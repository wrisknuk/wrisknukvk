package com.wrisknuk.wkontakte;

import android.graphics.Bitmap;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.TextView;
import java.util.List;

public class WallAdapter extends BaseAdapter {
    private final List<WallApi.WallPost> posts;

    public WallAdapter(List<WallApi.WallPost> posts) {
        this.posts = posts;
    }

    @Override
    public int getCount() { return posts.size(); }

    @Override
    public Object getItem(int position) { return posts.get(position); }

    @Override
    public long getItemId(int position) { return position; }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        View v = convertView;
        if (v == null) {
            v = android.view.LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.post_item, parent, false);
        }
        WallApi.WallPost p = posts.get(position);
        TextView tvName = v.findViewById(R.id.tvPostName);
        TextView tvText = v.findViewById(R.id.tvPostText);
        TextView tvTime = v.findViewById(R.id.tvPostTime);
        ImageView ivPic = v.findViewById(R.id.ivPostPic);

        String author = p.name.isEmpty() ? "@" + p.username : p.name;
        if (author.isEmpty()) author = "Пользователь";
        tvName.setText(author);

        if (p.text == null || p.text.isEmpty()) {
            tvText.setVisibility(View.GONE);
        } else {
            tvText.setVisibility(View.VISIBLE);
            tvText.setText(p.text);
        }

        tvTime.setText(PikApi.formatTime(p.createdAt));

        if (p.image != null && !p.image.isEmpty()) {
            ivPic.setVisibility(View.VISIBLE);
            Bitmap bmp = WallApi.decodeDataUrl(p.image);
            if (bmp != null) ivPic.setImageBitmap(bmp);
        } else {
            ivPic.setVisibility(View.GONE);
        }
        return v;
    }
}